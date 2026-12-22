package com.faire.catalogs.product_change_history.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import org.joda.money.CurrencyUnit

internal object ProductOptionPriceCurrencyQueries {
    fun getCurrencyById(
        session: ReadSession,
        productOptionPriceId: Id<DbCatalogProductOptionPrice>,
    ): CurrencyUnit? {
        return session.get(DbCatalogProductOptionPrice::class.java, productOptionPriceId)?.currency
    }
}
