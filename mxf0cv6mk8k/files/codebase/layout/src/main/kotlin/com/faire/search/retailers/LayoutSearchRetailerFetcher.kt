package com.faire.search.retailers

import com.faire.address.from
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.StateOrProvince
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class LayoutSearchRetailerFetcher @Inject constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : SearchRetailerFetcher {
    private val cache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(12L),
        cacheName = "LayoutRetailerCache",
        keyTypeLiteral = object : TypeLiteral<Token<RETAILER>>() {},
        valueTypeLiteral = object : TypeLiteral<SearchRetailer>() {},
        batchLoadFunction = ::load,
        maximumSize = 100_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.SEARCH,
    )

    private fun load(retailerTokens: Set<Token<RETAILER>>): Map<Token<RETAILER>, SearchRetailer> {
        return transactor.callReplicaReadOnly { session ->
            RetailerQueries.findByTokens(session, retailerTokens).associateBy(
                keySelector = { it.token },
                valueTransform = { dbRetailer ->
                    SearchRetailer(
                        token = dbRetailer.token,
                        stateForInsider = dbRetailer.bestAddressState?.name ?: dbRetailer.insiderExperimentState?.name,
                        latestMembershipVersion = dbRetailer.latestMembershipVersion,
                        latestMembershipState = dbRetailer.latestMembershipState,
                        latestMembershipFreeShippingAll = dbRetailer.latestMembershipFreeShippingAll,
                        country = dbRetailer.country,
                        bestAddress = SearchRetailer.BestAddress(
                            country = dbRetailer.bestAddressCountry,
                            state = dbRetailer.bestAddressState,
                            postalCode = dbRetailer.bestAddressPostalCode,
                            latLong = null,
                            stateOrProvince = dbRetailer.bestAddressState?.let {
                                StateOrProvince.from(it.name, it.country())
                            },
                        ),
                        identityConfirmed = dbRetailer.identityConfirmed,
                        createdAt = dbRetailer.createdAt,
                        isOnlineOnly = dbRetailer.isOnlineOnly(),
                        isSocialSeller = dbRetailer.isSocialSeller,
                        isReseller = dbRetailer.isReseller,
                        lastOrderAt = dbRetailer.lastOrderAt,
                        firstOrderAt = null,
                        currency = dbRetailer.currency,
                        emailAddress = dbRetailer.emailAddress,
                        blacklisted = dbRetailer.blacklisted,
                    )
                },
            )
        }
    }

    override fun getSearchRetailer(retailerToken: Token<RETAILER>): SearchRetailer? {
        return cache.get(retailerToken)
    }
}
