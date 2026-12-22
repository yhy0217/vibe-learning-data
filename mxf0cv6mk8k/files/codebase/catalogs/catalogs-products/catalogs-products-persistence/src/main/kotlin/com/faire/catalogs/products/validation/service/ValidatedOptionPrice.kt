package com.faire.catalogs.products.validation.service

import com.faire.address.toPriceGeoConstraint
import com.faire.common.toCurrencyUnit
import com.faire.core.money.moneyOf
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.PriceGeoConstraint
import org.joda.money.CurrencyUnit

sealed interface ValidatedOptionPrice {
    val priceGeoConstraint: PriceGeoConstraint

    /**
     * A structured representation of deleting a price on a Product Option
     */
    data class Delete(
        override val priceGeoConstraint: PriceGeoConstraint,
    ) : ValidatedOptionPrice

    /**
     * A structured wholesale/retail price for a Product Option
     */
    data class Update(
        override val priceGeoConstraint: PriceGeoConstraint,
        val wholesalePriceMinor: ULong,
        val retailPriceMinor: ULong,
        val currency: CurrencyUnit,
    ) : ValidatedOptionPrice {
        fun wholesalePrice(): FaireMoney = moneyOf(wholesalePriceMinor.toLong(), currency)
        fun retailPrice(): FaireMoney = moneyOf(retailPriceMinor.toLong(), currency)
    }
}

/**
 * Function for converting well-formed [Price]s to [ValidatedOptionPrice]s
 * Only works for well-formed data
 */
fun ProductOption.Price.toValidated(): ValidatedOptionPrice {
    require(wholesalePrice!!.currency == retailPrice!!.currency)
    return ValidatedOptionPrice.Update(
        priceGeoConstraint = geoConstraint!!.toPriceGeoConstraint(),
        wholesalePriceMinor = wholesalePrice!!.amountCents!!.toULong(),
        retailPriceMinor = retailPrice!!.amountCents!!.toULong(),
        currency = wholesalePrice!!.currency!!.toCurrencyUnit()!!,
    )
}
