package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.persistence.RetailerBrandVisitQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_BRANDS = 5

/**
 * Producer that fetches recently visited brands with their data for empty state suggestions.
 */
@Singleton
internal class EmptyStateBrandVisitsProducer @Inject constructor(
    private val transactor: Transactor,
    private val wireCache: WireCache,
) : Producer {
    @Produces
    fun produce(retailerToken: Token<RETAILER>): EmptyStateBrandDataResult {
        val brandVisits = transactor.callReplicaReadOnly { session ->
            RetailerBrandVisitQueries.getMostRecentVisitedBrandTokensWithTimestamps(
                session,
                retailerToken,
            )
        }

        if (brandVisits.isEmpty()) {
            return EmptyStateBrandDataResult(
                brands = mapOf(),
                timestamps = mapOf(),
            )
        }

        val allBrands = wireCache.getBrandsByTokens(brandVisits.keys)
        val activeBrands = allBrands
            .filter { (_, brand) -> brand.active == true }
            .entries
            .sortedByDescending { brandVisits[it.key]?.millis }
            .take(MAX_BRANDS)
            .associate { it.key to it.value }

        return EmptyStateBrandDataResult(
            brands = activeBrands,
            timestamps = brandVisits.filterKeys { it in activeBrands }.mapValues { it.value.millis },
        )
    }
}

/**
 * Result containing brand data and their visit timestamps.
 */
data class EmptyStateBrandDataResult(
    val brands: Map<Token<BRAND>, LayoutBrand>,
    val timestamps: Map<Token<BRAND>, Long>,
)
