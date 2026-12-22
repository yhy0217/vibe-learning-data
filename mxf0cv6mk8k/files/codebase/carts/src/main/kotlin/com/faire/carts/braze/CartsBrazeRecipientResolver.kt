package com.faire.carts.braze

import com.faire.address.Country
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.persistence.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver.RecipientData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartsBrazeRecipientResolver @Inject constructor(
    private val transactor: Transactor,
) : BrazeRecipientResolver {
    override fun resolveForRetailer(retailerToken: Token<RETAILER>): RecipientData? {
        return transactor.callReplicaReadOnly { session ->
            val dbRetailer = RetailerQueries.findByToken(session, retailerToken)
            val ownerUser = dbRetailer.ownerUser ?: return@callReplicaReadOnly null
            val localeKey = ownerUser.localeKey ?: return@callReplicaReadOnly null
            toRecipientData(ownerUser.token, localeKey, dbRetailer.country)
        }
    }

    override fun resolveForRetailerUser(retailerToken: Token<RETAILER>, userToken: Token<USER>): RecipientData {
        return transactor.callReplicaReadOnly { session ->
            val dbRetailer = RetailerQueries.findByToken(session, retailerToken)
            val dbUser = UserQueries.findByToken(session, userToken)
            val localeKey = checkNotNull(dbUser.localeKey) {
                "User $userToken of retailer $retailerToken has no locale key"
            }
            toRecipientData(userToken, localeKey, localeKey.country ?: dbRetailer.country)
        }
    }

    override fun resolveForBrand(brandToken: Token<BRAND>): RecipientData? {
        error("Brand Braze recipient resolution is not supported in carts (brand=$brandToken)")
    }

    private fun toRecipientData(userToken: Token<USER>, localeKey: LocaleKey, country: Country): RecipientData {
        return RecipientData(
            userToken = userToken,
            localeKey = localeKey,
            currencyLocaleKey = CurrencyLocaleKey.getCurrencyLocaleKeyFor(country, localeKey.language),
        )
    }
}
