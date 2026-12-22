package com.faire.catalogs.pricing_parity.email.service
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.comms_planner.braze.eventsender.BrazeRecipientResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.CurrencyLocaleKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * [BrazeRecipientResolver] for catalogs using replicated brand/owner data. Retailer flows are unsupported because
 * catalogs does not replicate retailer entities needed for resolution.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class CatalogsBrazeRecipientResolver @Inject constructor(
    private val transactor: Transactor,
) : BrazeRecipientResolver {

    override fun resolveForRetailer(retailerToken: Token<RETAILER>): BrazeRecipientResolver.RecipientData? {
        error(
            "Retailer Braze recipient resolution is not supported in catalogs (retailer=$retailerToken)",
        )
    }

    override fun resolveForRetailerUser(
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
    ): BrazeRecipientResolver.RecipientData {
        error(
            "Retailer Braze recipient resolution is not supported in catalogs (retailer=$retailerToken user=$userToken)",
        )
    }

    override fun resolveForBrand(brandToken: Token<BRAND>): BrazeRecipientResolver.RecipientData? {
        return transactor.callReplicaReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            val dbOwner = dbBrand.owner ?: return@callReplicaReadOnly null
            val localeKey = dbOwner.localeKey ?: return@callReplicaReadOnly null
            val currencyLocaleKey = CurrencyLocaleKey.getCurrencyLocaleKeyFor(
                dbBrand.shipsFromCountry(),
                localeKey.language,
            )
            BrazeRecipientResolver.RecipientData(
                userToken = dbOwner.token,
                localeKey = localeKey,
                currencyLocaleKey = currencyLocaleKey,
            )
        }
    }
}
