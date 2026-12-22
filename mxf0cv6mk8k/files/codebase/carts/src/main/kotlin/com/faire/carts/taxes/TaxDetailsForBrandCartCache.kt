package com.faire.carts.taxes

import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.TaxDetailQueries
import com.faire.carts.proto.TaxDetail
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.mapToSet
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.CART_SUMMARY_TAX_DETAILS_CACHE_TTL_SECONDS
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val CACHE_NAME = "TaxDetailsForBrandCartCache"

/**
 * Redis-backed loading cache for tax details associated with a brand cart.
 * Key: (cartToken, brandToken) → List<TaxDetail>
 *
 * On cache miss, loads tax details by fetching all active cart item tokens
 * for the brand cart, then querying the cart_item_tax_details join table.
 *
 * Cache is invalidated/set on write when [TaxDetailsService.setTaxDetails] is called.
 */
@Singleton
@TagProductArea(ProductArea.DUTIES)
internal class TaxDetailsForBrandCartCache @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    fun getTaxDetailsForBrandCarts(
        cartToken: Token<CART>,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, List<TaxDetail>> {
        val cacheKeys = brandTokens.mapToSet { TaxDetailsForBrandCartCacheKey(cartToken, it) }
        val results = cache.getAll(cacheKeys)
        return results.mapKeys { (key, _) -> key.brandToken }
    }

    fun setTaxDetailsForBrandCart(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        taxDetails: List<TaxDetail>,
    ) {
        val cacheKey = TaxDetailsForBrandCartCacheKey(cartToken, brandToken)
        cache.set(cacheKey, taxDetails)
    }

    private fun loadTaxDetailsForBrandCart(
        keys: Set<TaxDetailsForBrandCartCacheKey>,
    ): Map<TaxDetailsForBrandCartCacheKey, List<TaxDetail>> {
        if (keys.isEmpty()) return mapOf()

        return transactor.callPrimaryReadOnly { session ->
            val keysByCartToken = keys.groupBy { it.cartToken }

            val taxDetailsByCacheKey = keysByCartToken.flatMap { (cartToken, keysForCart) ->
                val brandTokens = keysForCart.map { it.brandToken }

                val cartItemTokensByBrand = CartItemQueries.getCartItemTokensForBrands(
                    session = session,
                    cartToken = cartToken,
                    brandTokens = brandTokens,
                )

                val taxDetailsByCartItem = TaxDetailQueries.findWiredCartsTaxDetailsByCartItemTokens(
                    session = session,
                    cartToken = cartToken,
                    cartItemTokens = cartItemTokensByBrand.values.flatten(),
                )

                return@flatMap keysForCart.map { key ->
                    val brandCartItemTokens = cartItemTokensByBrand[key.brandToken].orEmpty()
                    val taxDetailsForBrandCart = brandCartItemTokens.flatMap { cartItemToken ->
                        taxDetailsByCartItem[cartItemToken].orEmpty()
                    }
                    key to taxDetailsForBrandCart
                }
            }.toMap()

            return@callPrimaryReadOnly taxDetailsByCacheKey
        }
    }

    private val cacheExpiration: Duration
        get() = Duration.ofSeconds(settings.get(CART_SUMMARY_TAX_DETAILS_CACHE_TTL_SECONDS))

    private val cache = redisOnlyCacheProvider.getRedisLoadingCache(
        cacheName = CACHE_NAME,
        expireAfter = cacheExpiration,
        valueTypeLiteral = typeLiteral(),
        loader = ::loadTaxDetailsForBrandCart,
        cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.DUTIES,
    )
}

private data class TaxDetailsForBrandCartCacheKey(
    val cartToken: Token<CART>,
    val brandToken: Token<BRAND>,
)
