package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.scope.ActionScopedProvider
import org.joda.money.CurrencyUnit
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

internal data class BrandCatalogCurrency(val currencyUnit: CurrencyUnit)

@Singleton
internal class BrandCatalogCurrencyProvider @Inject constructor(
    private val brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    private val transactor: Transactor,
) : ActionScopedProvider<BrandCatalogCurrency> {

    override fun get(): BrandCatalogCurrency {
        val brandToken = brandTokenProvider.getIfInScope()?.getOrNull()
        if (brandToken == null) {
            logger.warn("Current user is not associated with a brand, defaulting catalog currency to USD")
            return BrandCatalogCurrency(CurrencyUnit.USD)
        }
        return transactor.callReplicaReadOnly { session ->
            val dbBrand = BrandQueries.findByToken(session, brandToken)
            BrandCatalogCurrency(dbBrand.shopCurrency)
        }
    }
}
