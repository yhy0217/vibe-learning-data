package com.faire.shipping.pallet_shipping.persistence.retailer_preferences

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

/**
 * Every lookup here is keyed by address token, which is unique on the table. Callers pass at most one
 * API list of addresses (`RetailerAddressPalletPreferenceList.preferences`, maxSize 50), so a single
 * call reads at most 50 rows; nothing lists a retailer's rows unbounded.
 */
object RetailerAddressPalletPreferenceQueries :
    EntityQueries<DbRetailerAddressPalletPreference>(DbRetailerAddressPalletPreference::class.java) {

    fun singleOrNullByAddressToken(
        session: ReadSession,
        addressToken: Token<ADDRESS>,
    ): DbRetailerAddressPalletPreference? {
        return session.createYawnCriteria(DbRetailerAddressPalletPreferenceTable) { preferences ->
            addEq(preferences.addressToken, addressToken)
        }.uniqueResult()
    }

    fun listByAddressTokens(
        session: ReadSession,
        addressTokens: Collection<Token<ADDRESS>>,
    ): List<DbRetailerAddressPalletPreference> {
        if (addressTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbRetailerAddressPalletPreferenceTable) { preferences ->
            addIn(preferences.addressToken, addressTokens)
        }.list()
    }
}
