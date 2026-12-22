package com.faire.carts.producers

import com.faire.carts.BrandCartDetails
import com.faire.carts.persistence.BrandCartDetailsQueries
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PersistedBrandCartDetailsProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        paginatedBrandCartsData: PaginatedBrandCartsData,
    ): Map<Token<BRAND_CART>, BrandCartDetails> {
        val brandCartTokens = paginatedBrandCartsData.brandCarts.mapNotNull { it.brandCart?.token?.toToken<BRAND_CART>() }
            .takeIf { it.isNotEmpty() }
            ?: return mapOf()

        return transactor.callPrimaryReadOnly { session ->
            BrandCartDetailsQueries.listByTokens(session, brandCartTokens)
                .associate { it.brandCartToken to it.toBrandCartDetails() }
        }
    }
}
