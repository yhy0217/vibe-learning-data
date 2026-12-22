package com.faire.catalogs.products.service

import com.faire.api.DataUpdateStrategy
import com.faire.api.DataUpdateStrategy.REPLACE
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.catalogs.products.validation.service.ValidatedOptionPrice
import com.faire.persistence.WriteSession
import com.faire.proto.geo.PriceGeoConstraint
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductOptionPriceManager @Inject constructor(
    private val dbPriceFactory: DbCatalogProductOptionPrice.Factory,
) {
    fun createOrUpdatePrices(
        session: WriteSession,
        dbOption: DbCatalogProductOption,
        prices: Map<PriceGeoConstraint, ValidatedOptionPrice>,
        method: DataUpdateStrategy,
    ) {
        if (method == REPLACE) {
            dbOption.deleteAllPrices(session)
        }

        for (price in prices.values) {
            when (price) {
                is ValidatedOptionPrice.Delete -> dbOption.deletePrice(session, price.priceGeoConstraint)
                is ValidatedOptionPrice.Update -> createOrUpdatePrice(
                    session = session,
                    productOption = dbOption,
                    price = price,
                )
            }
        }
    }

    private fun createOrUpdatePrice(
        session: WriteSession,
        productOption: DbCatalogProductOption,
        price: ValidatedOptionPrice.Update,
    ): DbCatalogProductOptionPrice {
        return productOption.addOrUpdatePrice(
            session = session,
            priceGeoConstraint = price.priceGeoConstraint,
            wholesalePriceMinor = price.wholesalePrice().amountCents!!,
            retailPriceMinor = price.retailPrice().amountCents!!,
            currency = price.currency,
            dbPriceFactory = dbPriceFactory,
        )
    }
}
