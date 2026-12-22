// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.ProductTaxProfileData
import com.faire.common.ReducedTaxRate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.TaxConfiguration
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.TAXES)
internal class BackendProductTaxProfileReader @Inject internal constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : ProductTaxProfileReader {

    private val taxProfilesByProductOptionCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofMinutes(60L),
        cacheName = "ProductOptionTaxProfileDataCache",
        valueTypeLiteral = object : TypeLiteral<ProductTaxProfileData>() {},
        batchLoadFunction = ::loadTaxProfilesForOptions,
        maximumSize = CaffeineProvider.DEFAULT_MAX_SIZE,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.TAXES,
    )

    override fun getTaxConfigurationForProduct(product: Product): TaxConfiguration? {
        val firstProductOptionToken = product.options.firstOrNull()?.token?.toToken<PRODUCT_OPTION>() ?: return null
        return taxProfilesByProductOptionCache.get(firstProductOptionToken).toTaxConfiguration()
    }

    override fun getTaxProfilesForOptions(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductTaxProfileData> {
        return taxProfilesByProductOptionCache.getAll(productOptionTokens)
    }

    override fun getReducedRatesForOptions(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, List<ReducedTaxRate>> {
        return getTaxProfilesForOptions(productOptionTokens).mapValues { it.value.reducedRates }
    }

    override fun invalidateReducedRatesForOptions(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ) {
        if (productOptionTokens.isNotEmpty()) {
            taxProfilesByProductOptionCache.invalidateAll(productOptionTokens)
        }
    }

    private fun loadTaxProfilesForOptions(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductTaxProfileData> {
        val profilesByProductOptionToken = transactor.callReplicaReadOnly { session ->
            ProductOptionTaxProfileQueries.findTaxProfilesByProductOptionTokens(
                session = session,
                productOptionTokens = productOptionTokens,
            )
        }
        val missingProductOptionTokens = productOptionTokens - profilesByProductOptionToken.keys
        return profilesByProductOptionToken + missingProductOptionTokens.associateWith { ProductTaxProfileData.STANDARD }
    }
}
