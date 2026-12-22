// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.brand.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class BackendDefaultBrandPriceServiceDataLoader @Inject constructor(
    private val transactor: Transactor,
) : DefaultBrandPriceService.DataLoader {
    override fun getBrandShopCurrency(brandToken: Token<BRAND>): CurrencyUnit {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            dbBrand.shopCurrency
        }
    }
}
