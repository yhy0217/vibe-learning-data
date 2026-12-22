package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.BrandTokensRetrievalParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.NonPaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.filter_sections.FilterArguments
import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.persistence.Cursor
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.EncodedCursor
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartWithoutItemsField
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PaginatedBrandCartsProducer @Inject internal constructor(
    private val gson: Gson,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : Producer {
    @Produces
    fun produces(
        validatedGetCartRequest: ValidatedGetCartRequest,
        filterArguments: FilterArguments,
    ): PaginatedBrandCartsData {
        return transactor.callPrimaryReadOnly { session ->
            val queryResults = when (val retrievalParams = validatedGetCartRequest.retrievalParams) {
                is PaginatedFilteredBrandCartRetrievalParams -> {
                    val decodedCursor = retrievalParams.cursor?.let { EncodedCursor(it).decode<Cursor>(gson) }
                    val savedForLater = when {
                        retrievalParams.savedForLater != null -> retrievalParams.savedForLater
                        filterArguments.onlySavedForLater -> true
                        else -> null
                    }
                    BrandCartQueries.getPaginatedBrandCarts(
                        session = session,
                        cartToken = validatedGetCartRequest.cartToken,
                        savedForLater = savedForLater,
                        hasFbfBenefits = retrievalParams.hasFbfBenefits,
                        cursor = decodedCursor,
                        maxResults = retrievalParams.maxResults,
                        includeAutoRemovedBrandCarts = true,
                        filterArguments = filterArguments,
                    )
                }
                is NonPaginatedFilteredBrandCartRetrievalParams -> {
                    BrandCartQueries.getDbBrandCarts(
                        session = session,
                        cartToken = validatedGetCartRequest.cartToken,
                        brandTokens = setOf(),
                        sortBrandCartsBy = validatedGetCartRequest.sortBrandCartsBy,
                        savedForLater = retrievalParams.savedForLater,
                        hasFbfBenefits = retrievalParams.hasFbfBenefits,
                    )
                }
                is BrandTokensRetrievalParams -> {
                    BrandCartQueries.getDbBrandCarts(
                        session = session,
                        cartToken = validatedGetCartRequest.cartToken,
                        brandTokens = retrievalParams.brandTokens,
                        sortBrandCartsBy = validatedGetCartRequest.sortBrandCartsBy,
                        savedForLater = null,
                        hasFbfBenefits = null,
                    )
                }
            }

            PaginatedBrandCartsData(
                brandCarts = queryResults.dbBrandCarts.distinctBy { it.brandToken }.map { wireAdapter.toWire(it) },
                nextCursor = queryResults.cursor?.let { EncodedCursor.encode(gson, it).value },
                brandTokensWithActiveRemovals = queryResults.dbBrandCarts
                    .filter { it.hasActiveRemovalResolution }
                    .mapToSet { it.brandToken },
            )
        }
    }

    data class PaginatedBrandCartsData(
        val brandCarts: List<BrandCartWithoutItemsField>,
        val nextCursor: String?,
        val brandTokensWithActiveRemovals: Set<Token<BRAND>>,
    )
}
