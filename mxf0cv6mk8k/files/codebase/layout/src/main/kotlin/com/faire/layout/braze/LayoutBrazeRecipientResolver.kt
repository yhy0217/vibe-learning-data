package com.faire.layout.braze

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver.RecipientData
import com.faire.layout.persistence.LayoutUserQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.localization.CurrencyLocaleKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrazeRecipientResolver @Inject constructor(
    private val transactor: Transactor,
) : BrazeRecipientResolver {
    override fun resolveForRetailer(retailerToken: Token<RETAILER>): RecipientData? {
        return transactor.callReplicaReadOnly { session ->
            val dbRetailer = RetailerQueries.findByTokenOrNull(session, retailerToken)
                ?: return@callReplicaReadOnly null
            val ownerUserToken = dbRetailer.ownerUserToken ?: return@callReplicaReadOnly null
            val localeKey = LayoutUserQueries.findLocaleKeyByUserToken(session, ownerUserToken)
                ?: return@callReplicaReadOnly null

            RecipientData(
                userToken = ownerUserToken,
                localeKey = localeKey,
                currencyLocaleKey = CurrencyLocaleKey.getCurrencyLocaleKeyFor(
                    dbRetailer.country,
                    localeKey.language,
                ),
            )
        }
    }

    override fun resolveForRetailerUser(
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
    ): RecipientData {
        error("not supported")
    }

    override fun resolveForBrand(brandToken: Token<BRAND>): RecipientData? {
        return null
    }
}
