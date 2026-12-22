package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.producers.qualifiers.IsSavedForLaterFaireSourceEnabled
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Similar to [PaginatedBrandCartsProducer], but fetches all of the Faire Source carts.
 *
 * Does not do pagination. As of November 2025, we have few enough brands that are Faire Source enabled that
 * the list will not be too long.
 */
@Singleton
internal class FaireSourceBrandCartsProducer @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : Producer {
    /**
     * Purposely ignores the query string, because we're checking in a separate node whether any of the brand carts
     * match the query.
     * In this one, we fetch all Faire Source brand carts, because if any of them match in the other query we need them all
     * anyways.
     */
    @Produces
    fun produces(
        validatedGetCartRequest: ValidatedGetCartRequest,
        @IsSavedForLaterFaireSourceEnabled includeSavedForLater: Boolean,
    ): PaginatedBrandCartsProducer.PaginatedBrandCartsData {
        val queryResults = transactor.callPrimaryReadOnly { session ->
            BrandCartQueries.getDbBrandCartsForFbF(
                session = session,
                cartToken = validatedGetCartRequest.cartToken,
                sortBrandCartsBy = validatedGetCartRequest.sortBrandCartsBy,
                includeSavedForLater = includeSavedForLater,
            )
        }
        return PaginatedBrandCartsProducer.PaginatedBrandCartsData(
            brandCarts = queryResults.dbBrandCarts.distinctBy { it.brandToken }.map { wireAdapter.toWire(it) },
            nextCursor = null,
            brandTokensWithActiveRemovals = queryResults.dbBrandCarts
                .filter { it.hasActiveRemovalResolution }
                .mapToSet { it.brandToken },
        )
    }
}
