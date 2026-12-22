package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import com.faire.product.DefaultBrandPriceService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class CatalogsDefaultBrandPriceServiceDataLoader @Inject constructor(
    private val transactor: Transactor,
) : DefaultBrandPriceService.DataLoader {
    override fun getBrandShopCurrency(brandToken: Token<BRAND>): CurrencyUnit {
        return transactor.callPrimaryReadOnly { session ->
            BrandQueries.findByToken(session, brandToken).shopCurrency
        }
    }
}
