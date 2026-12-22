package com.faire.catalogs.products.endpoint

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.catalogs.persistence.queries.ProductCreationSourceQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.session.SessionDataProvider
import com.faire.persistence.Transactor
import com.faire.product.OwningBrandCache
import com.faire.proto.data.Product
import com.faire.settings.PredefinedTokensSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

/**
 * Loads products for ProductApi.batch's response.
 */
@Singleton
internal class ProductBatchApiHelper @Inject constructor(
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
    private val wireAdapter: WireAdapter,
    private val brandTokenProvider: ActionScoped<Optional<Token<BRAND>>>,
    private val owningBrandCache: OwningBrandCache,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) {
    fun getProducts(
        productTokens: List<Token<PRODUCT>>,
        includeCreationSource: Boolean = false,
    ): List<Product> {
        ensureCurrentUserHasAccessToRequestedProducts(productTokens)

        return transactor.callPrimaryReadOnly { session ->
            val dbProducts = productFetcher.findByTokens(session, productTokens).filter { !it.states.isDeleted }
            val products = wireAdapter.toWire(dbProducts)

            if (!includeCreationSource || products.isEmpty()) {
                return@callPrimaryReadOnly products
            }

            val creationSources = ProductCreationSourceQueries.findCreationSourceForProducts(
                session = session,
                productTokens = productTokens,
            )

            products.map { product ->
                val productToken = product.token?.toToken<PRODUCT>()
                val creationSource = productToken?.let { token -> creationSources[token] }
                product.copy(createdWith = creationSource?.createdWith)
            }
        }
    }

    private fun ensureCurrentUserHasAccessToRequestedProducts(productTokens: List<Token<PRODUCT>>) {
        val brandToken = brandTokenProvider.getIfInScope()?.getOrNull()
        // if brand token is not linked to session, admin can still access
        if (brandToken === null) {
            val sessionData = sessionDataProvider.get()
            if (sessionData?.isAdmin == true) {
                return
            }
            throw unauthorized()
        }

        // Sale Collections fulfills flash sales for other brands, so its warehouse users must read their products
        if (brandToken.id == settings.get(PredefinedTokensSetting.MAKER_MARKET_BRAND_TOKEN)) return

        val productsBrandTokens = owningBrandCache.getOwningBrands(productTokens).values
        if (productsBrandTokens.any { it != brandToken }) {
            throw notFound()
        }
    }
}
