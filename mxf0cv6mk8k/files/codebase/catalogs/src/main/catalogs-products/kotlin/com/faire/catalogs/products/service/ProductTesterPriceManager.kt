package com.faire.catalogs.products.service

import com.faire.address.Country
import com.faire.address.toPriceGeoConstraint
import com.faire.api.DataUpdateStrategy
import com.faire.api.DataUpdateStrategy.MERGE
import com.faire.api.DataUpdateStrategy.REPLACE
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductTesterPrice
import com.faire.common.associateByMutable
import com.faire.core.money.currencyUnit
import com.faire.persistence.WriteSession
import com.faire.product.toProductPriceCountryGroup
import com.faire.proto.data.ProductTesterPrice
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductTesterPriceManager @Inject constructor(
    private val dbProductTesterPriceFactory: DbCatalogProductTesterPrice.Factory,
) {

    fun createOrUpdateTesterPricesWithReplace(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        testerPrices: List<ProductTesterPrice>,
    ) {
        createOrUpdateTesterPrices(session, dbProduct, testerPrices, REPLACE)
    }

    fun createOrUpdateTesterPricesWithMerge(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        testerPrices: List<ProductTesterPrice>,
    ) {
        createOrUpdateTesterPrices(session, dbProduct, testerPrices, MERGE)
    }

    private fun createOrUpdateTesterPrices(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        testerPrices: List<ProductTesterPrice>,
        method: DataUpdateStrategy,
    ) {
        val currentTesterPricesByGeoConstraint =
            dbProduct.allTesterPrices.associateBy { Pair(it.country, it.countryGroup) }
        val pricesToUpsertByGeoConstraint = testerPrices.associateByMutable { price ->
            Pair(
                price.geoConstraint?.country?.let { Country.fromIsoCode(it) },
                price.geoConstraint?.countryGroup?.toProductPriceCountryGroup(),
            )
        }

        for ((geoConstraint, currentTesterPrice) in currentTesterPricesByGeoConstraint) {
            val priceToUpdate = pricesToUpsertByGeoConstraint[geoConstraint]

            // A new value was passed for an existing amount. Let's update it.
            if (priceToUpdate != null) {
                currentTesterPrice.amountMinor = priceToUpdate.testerPrice!!.amountCents!!
                currentTesterPrice.currency = priceToUpdate.testerPrice!!.currencyUnit()
                currentTesterPrice.deleted = false

                // Since we used this value to update the existing amount, we can remove it from the list
                pricesToUpsertByGeoConstraint.remove(geoConstraint)
            } else if (method == REPLACE) {
                // No new value was received for this amount, so lets soft deleted it
                currentTesterPrice.deleted = true
            }

            session.update(currentTesterPrice)
        }

        for (newPrice in pricesToUpsertByGeoConstraint.values) {
            val dbProductTesterPrice = dbProductTesterPriceFactory.create(
                session = session,
                priceGeoConstraint = newPrice.geoConstraint!!.toPriceGeoConstraint(),
                price = newPrice.testerPrice!!,
                dbProduct = dbProduct,
            )

            dbProduct.allTesterPrices.add(dbProductTesterPrice)
            session.save(dbProductTesterPrice)
        }
    }
}
