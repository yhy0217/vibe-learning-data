package com.faire.carts.persistence

import com.faire.carts.pricing.CartProductCustomizationPriceProvider
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.money.currencyUnit
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ItemCustomizationChargeRepricer @Inject constructor(
    private val wireAdapter: WireAdapter,
    private val customizationPriceProvider: CartProductCustomizationPriceProvider,
) {
    fun repriceForRetailer(session: WriteSession, dbCart: DbCart, retailerToken: Token<RETAILER>) {
        val dbItemCustomizations = dbCart.getItems().flatMap { it.customizations }
        val retailerCountry = RetailerQueries.findByTokenOrNull(session, retailerToken)?.country
        if (retailerCountry == null || dbItemCustomizations.isEmpty()) {
            return
        }

        val productCustomizations = ProductCustomizationQueries
            .findByTokens(session, dbItemCustomizations.mapToSet { it.productCustomizationToken })
            .map { it.toCartProductCustomization(wireAdapter) }
            .filter { it.additionalCharges.isNotEmpty() }
        if (productCustomizations.isEmpty()) {
            return
        }
        val charges = customizationPriceProvider.get(
            productCustomizations = productCustomizations,
            retailerCountry = retailerCountry,
        )

        for (dbItemCustomization in dbItemCustomizations) {
            val charge = charges[dbItemCustomization.productCustomizationToken] ?: continue
            dbItemCustomization.additionalChargeAmountCents = charge.amountCents!!
            dbItemCustomization.currency = charge.currencyUnit()
            session.update(dbItemCustomization)
        }
    }
}
