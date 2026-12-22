package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.filter_sections.FilterArguments
import com.faire.carts.persistence.BrandCartQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.CartV2.CartStats
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartStatsProducer @Inject internal constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        validatedGetCartRequest: ValidatedGetCartRequest,
        filterArguments: FilterArguments,
    ): CartStats? {
        if (validatedGetCartRequest.retrievalParams !is PaginatedFilteredBrandCartRetrievalParams) {
            return null
        }
        return transactor.callPrimaryReadOnly { session ->
            val totalBrandCounts = BrandCartQueries.getTotalBrandCartsByState(
                session = session,
                cartToken = validatedGetCartRequest.cartToken,
                collaboratorUserTokens = filterArguments.collaboratorUserTokens,
                submittedForReview = filterArguments.submittedForReview,
                query = filterArguments.query,
                includeAutoRemovedBrandCarts = true,
            )

            val fbfBenefitsBrandCount = BrandCartQueries.getActiveBrandCartsWithFulfilledByFaireBenefitsCount(
                session = session,
                cartToken = validatedGetCartRequest.cartToken,
                collaboratorUserTokens = filterArguments.collaboratorUserTokens,
                submittedForReview = filterArguments.submittedForReview,
                query = filterArguments.query,
                includeAutoRemovedBrandCarts = true,
            )

            CartStats(
                activeBrandCount = totalBrandCounts[BrandCart.State.ACTIVE] ?: 0,
                savedForLaterBrandCount = totalBrandCounts[BrandCart.State.SAVED_FOR_LATER] ?: 0,
                fulfilledByFaireBenefitsCount = fbfBenefitsBrandCount,
            )
        }
    }
}
