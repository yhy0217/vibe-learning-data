package com.faire.carts.producers

import com.faire.carts.PrepackPrices
import com.faire.common.mapNotNullToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.div
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.core.money.times
import com.faire.money.MoneyChanger
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.CART)

/**
 * Computes the aggregate [PrepackPrices] (total, retail, per-unit) for the cart items belonging
 * to a single prepack collection. Items denominated in a currency other than `priceCurrency`
 * are converted before summing — read-path defense for FD-309973, retiring once the write-path
 * fix and backfill are in.
 */
@Singleton
internal class PrepackPriceCalculator @Inject constructor(
    private val moneyChanger: MoneyChanger,
) {
    fun compute(
        cartItemsForCollection: List<CartItem>,
        prepackQuantity: Long,
        priceCurrency: String,
    ): PrepackPrices {
        if (prepackQuantity == 0L) {
            val zero = moneyOf(0, priceCurrency)
            return PrepackPrices(zero, zero, zero, zero, zero)
        }

        logMixedCurrencyIfApplicable(cartItemsForCollection, priceCurrency)

        val targetCurrencyUnit = CurrencyUnit.of(priceCurrency)

        val totalPrice = cartItemsForCollection.sumByFaireMoney(priceCurrency) { item ->
            moneyChanger.convert(item.price!!, targetCurrencyUnit) * item.quantity!!
        }
        val totalRetailPrice = cartItemsForCollection.sumByFaireMoney(priceCurrency) { item ->
            moneyChanger.convert(item.retailPrice!!, targetCurrencyUnit) * item.quantity!!
        }
        val totalUnitQuantity = cartItemsForCollection.sumOf { it.quantity!! }
        return PrepackPrices(
            price = totalPrice / prepackQuantity,
            retailPrice = totalRetailPrice / prepackQuantity,
            perUnitWholesalePrice = totalPrice / totalUnitQuantity,
            perUnitRetailPrice = totalRetailPrice / totalUnitQuantity,
            totalPrice = totalPrice,
        )
    }

    private fun logMixedCurrencyIfApplicable(
        cartItemsForCollection: List<CartItem>,
        priceCurrency: String,
    ) {
        val itemCurrencies = cartItemsForCollection.mapNotNullToSet { it.price?.currency }
        if (itemCurrencies.size <= 1 && itemCurrencies.singleOrNull() == priceCurrency) return

        val metadata = buildMap<String, Any> {
            put("priceCurrency", priceCurrency)
            put("itemCurrencies", itemCurrencies)
            put("cartItemTokens", cartItemsForCollection.mapNotNull { it.token })
            cartItemsForCollection.firstOrNull()?.productCollectionToken?.let { put("productCollectionToken", it) }
            cartItemsForCollection.firstOrNull()?.brandToken?.let { put("brandToken", it) }
        }
        logger.warn(
            "Prepack has mixed-currency cart items; converting to $priceCurrency before summing (FD-309973)",
            metadata,
        )
    }
}
