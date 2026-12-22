package com.faire.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.env.Env
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.persistence.StyleQuizQueries
import com.faire.persistence.Transactor
import com.faire.retailers.apparel.ApparelRetailerDefinition
import com.faire.retailers.apparel.ApparelRetailerUtils
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

/**
 * The global source of truth lives on the DS side. BE simply reads that data via Dynamo. Additionally,
 * the BE overrides that data when a retailer updates its store type.
 */
@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutApparelRetailerDefinition @Inject constructor(
    private val apparelRetailerUtils: ApparelRetailerUtils,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val transactor: Transactor,
    private val env: Env,
    caffeineProvider: CaffeineProvider,
) : ApparelRetailerDefinition {
    private val isApparelRetailerCache = caffeineProvider.getWithRedisCaching<Token<RETAILER>, Boolean>(
        expireAfter = Duration.ofHours(4),
        cacheName = "LayoutApparelRetailerDefinition.isApparelRetailerCache",
        valueTypeLiteral = object : TypeLiteral<Boolean>() {},
        batchLoadFunction = { retailerTokens ->
            loadAreApparelRetailers(
                retailerTokens = retailerTokens,
            )
        },
        maximumSize = 25_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.LAYOUT_SERVICE,
    )

    fun invalidateCache(retailerTokens: Collection<Token<RETAILER>>) {
        isApparelRetailerCache.invalidateAll(retailerTokens)
    }

    override fun isApparelRetailer(retailerToken: Token<RETAILER>): Boolean {
        val isApparel = actionScopedRequestInformation.getIfInScope()?.isApparelRetailerOverride
            ?: isApparelRetailerCache[retailerToken]
            ?: false

        return isApparel
    }

    private fun loadAreApparelRetailers(
        retailerTokens: Set<Token<RETAILER>>,
    ): Map<Token<RETAILER>, Boolean> {
        val storeTypes = transactor.callPrimaryReadOnly { session ->
            StyleQuizQueries.findStoreTypeByRetailerTokens(session, retailerTokens)
        }

        return apparelRetailerUtils.isRetailerApparel(
            retailerTokens,
            storeTypes,
            skipLocalCache = false,
            useDynamoDb = env.isProdOrStagingOrPrerelease,
        )
    }
}
