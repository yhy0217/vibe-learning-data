package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BrandCatalogCurrency
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import com.faire.product.GeoSpecificPricing
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.joda.money.CurrencyUnit
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

@Singleton
internal class BulkProductBrandCurrencyCalculator @Inject constructor(
    private val geoSpecificPricing: GeoSpecificPricing,
    private val brandCatalogCurrencyProvider: ActionScoped<BrandCatalogCurrency>,
    private val brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    private val transactor: Transactor,
) {
    fun get(useCountryCurrency: Boolean = false): CurrencyUnit {
        val brandToken = brandTokenProvider.getIfInScope()?.getOrNull() ?: return CurrencyUnit.USD

        val inferredCurrency = brandCatalogCurrencyProvider.get().currencyUnit
        return if (useCountryCurrency && inferredCurrency == CurrencyUnit.USD) {
            getCurrencyForCountry(brandToken)
        } else {
            inferredCurrency
        }
    }

    private fun getCurrencyForCountry(brandToken: Token<BRAND>): CurrencyUnit {
        val brandCountry = transactor.callReplicaReadOnly { session ->
            BrandQueries.findByToken(session, brandToken).basedIn
        }

        return brandCountry
            ?.let { geoSpecificPricing.getCurrencyForCountry(it) }
            ?: CurrencyUnit.USD
    }
}
