package com.faire.carts.producers

import com.faire.carts.BrandCartReviewEventType
import com.faire.carts.persistence.DbBrandCartReviewEventTable
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.producers.qualifiers.ShouldReturnCollaboratorsInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandCartReviewRequestProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        paginatedBrandCarts: PaginatedBrandCartsData,
        @ShouldReturnCollaboratorsInfo shouldReturnCollaboratorsInfo: Boolean,
    ): Map<Token<BRAND_CART>, Token<USER>> {
        if (!shouldReturnCollaboratorsInfo) return mapOf()

        val brandCartTokens = paginatedBrandCarts.brandCarts.mapNotNull { it.brandCart?.token?.toToken<BRAND_CART>() }
        if (brandCartTokens.isEmpty()) return mapOf()

        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandCartReviewEventTable) { reviewEvents ->
                addIn(reviewEvents.brandCartToken, brandCartTokens)
                addEq(reviewEvents.type, BrandCartReviewEventType.REVIEW)
                addIsNull(reviewEvents.cancelledAt)

                project(YawnProjections.pair(reviewEvents.brandCartToken, reviewEvents.userToken))
            }.list().associate { it.first to it.second }
        }
    }
}
