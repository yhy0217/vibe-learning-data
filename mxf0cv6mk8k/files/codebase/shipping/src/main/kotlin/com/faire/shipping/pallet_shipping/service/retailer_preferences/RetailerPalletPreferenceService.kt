package com.faire.shipping.pallet_shipping.service.retailer_preferences

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.RetailerPalletPreference
import com.faire.proto.data.RetailerPalletPreference.UNCONFIRMED
import com.faire.proto.shipping.RetailerAddressPalletPreference
import com.faire.proto.shipping.RetailerAddressPalletPreferenceList
import com.faire.shipping.pallet_shipping.persistence.retailer_preferences.DbRetailerAddressPalletPreference
import com.faire.shipping.pallet_shipping.persistence.retailer_preferences.RetailerAddressPalletPreferenceQueries
import com.faire.shipping.persistence.queries.ShippingAddressQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Reads and writes [DbRetailerAddressPalletPreference] rows. Both the preferences table and the replicated
 * `addresses` table used for ownership checks live only in shipping's CockroachDB store, so every call here
 * goes through the [CrdbReadWrite] transactor.
 */
@Singleton
internal class RetailerPalletPreferenceService @Inject constructor(
    @CrdbReadWrite private val transactor: Transactor,
) {
    fun getPalletPreference(addressToken: Token<ADDRESS>): RetailerPalletPreference {
        return transactor.callPrimaryReadOnly { session ->
            RetailerAddressPalletPreferenceQueries.singleOrNullByAddressToken(session, addressToken)?.palletPreference
                ?: UNCONFIRMED
        }
    }

    fun getPalletPreferences(retailerToken: Token<RETAILER>): RetailerAddressPalletPreferenceList {
        return transactor.callPrimaryReadOnly { session -> getPalletPreferences(session, retailerToken) }
    }

    fun updatePalletPreferences(
        retailerToken: Token<RETAILER>,
        updatedByUserToken: Token<USER>?,
        request: RetailerAddressPalletPreferenceList,
    ): RetailerAddressPalletPreferenceList {
        RetailerAddressPalletPreferenceRequestValidator.validate(request)

        return transactor.callPrimary { session ->
            for (entry in request.preferences) {
                val addressToken = entry.addressToken!!.toToken<ADDRESS>()
                ShippingAddressQueries.findActiveRetailerShippingAddress(session, retailerToken, addressToken)
                    ?: throw notFound()
                if (entry.preference != UNCONFIRMED) {
                    savePalletPreference(session, retailerToken, addressToken, entry.preference!!, updatedByUserToken)
                }
            }
            getPalletPreferences(session, retailerToken)
        }
    }

    private fun getPalletPreferences(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): RetailerAddressPalletPreferenceList {
        val dbAddresses = ShippingAddressQueries.listActiveForRetailer(
            session = session,
            retailerToken = retailerToken,
            maxResults = RetailerAddressPalletPreferenceRequestValidator.MAX_PREFERENCES,
        )
        val preferencesByAddressToken = RetailerAddressPalletPreferenceQueries
            .listByAddressTokens(session, dbAddresses.map { it.token })
            .associate { it.addressToken to it.palletPreference }
        val preferences = dbAddresses.map { dbAddress ->
            RetailerAddressPalletPreference(
                addressToken = dbAddress.token.id,
                preference = preferencesByAddressToken[dbAddress.token] ?: UNCONFIRMED,
            )
        }
        return RetailerAddressPalletPreferenceList(preferences = preferences)
    }

    private fun savePalletPreference(
        session: WriteSession,
        retailerToken: Token<RETAILER>,
        addressToken: Token<ADDRESS>,
        palletPreference: RetailerPalletPreference,
        updatedByUserToken: Token<USER>?,
    ) {
        val existing = RetailerAddressPalletPreferenceQueries.singleOrNullByAddressToken(session, addressToken)
        if (existing == null) {
            DbRetailerAddressPalletPreference.Factory.create(
                session = session,
                retailerToken = retailerToken,
                addressToken = addressToken,
                palletPreference = palletPreference,
                updatedByUserToken = updatedByUserToken,
            )
        } else {
            existing.update(session, palletPreference, updatedByUserToken)
        }
    }
}
