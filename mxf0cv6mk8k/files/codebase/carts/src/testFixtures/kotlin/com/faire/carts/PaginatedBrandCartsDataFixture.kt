package com.faire.carts

import com.faire.carts.producers.PaginatedBrandCartsProducer
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toDateTime
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartWithoutItemsField
import com.faire.proto.data.FulfilledByFaireBenefitsType
import java.util.UUID

internal object PaginatedBrandCartsDataFixture {
    fun create(
        brandTokens: List<Token<TokenType.BRAND>>,
        savedForLater: Boolean = false,
        includeCursor: Boolean = false,
        includeRequestedShipDates: Boolean = false,
        fulfilledByFaireBenefits: Map<Token<TokenType.BRAND>, FulfilledByFaireBenefitsType> = mapOf(),
        brandTokensWithActiveRemovals: Set<Token<TokenType.BRAND>> = setOf(),
    ): PaginatedBrandCartsProducer.PaginatedBrandCartsData {
        val brandCarts = mutableListOf<BrandCartWithoutItemsField>()

        val state = if (savedForLater) BrandCart.State.SAVED_FOR_LATER else BrandCart.State.ACTIVE

        for ((index, brandToken) in brandTokens.withIndex()) {
            brandCarts.add(
                createBrandCartWithoutItemsField(
                    state,
                    brandToken,
                    includeRequestedShipDates,
                    index,
                    fulfilledByFaireBenefitsType = fulfilledByFaireBenefits[brandToken],
                ),
            )
        }

        val nextCursor = if (includeCursor) {
            UUID.randomUUID().toString()
        } else {
            null
        }

        return PaginatedBrandCartsProducer.PaginatedBrandCartsData(
            brandCarts = brandCarts,
            nextCursor = nextCursor,
            brandTokensWithActiveRemovals = brandTokensWithActiveRemovals,
        )
    }

    private fun createBrandCartWithoutItemsField(
        state: BrandCart.State,
        brandToken: Token<TokenType.BRAND>,
        includeRequestedShipDates: Boolean,
        index: Int,
        fulfilledByFaireBenefitsType: FulfilledByFaireBenefitsType?,
    ): BrandCartWithoutItemsField {
        val requestedShipDate = if (includeRequestedShipDates) {
            1700000000000L.toDateTime().plusMinutes(index)
        } else {
            null
        }

        val brandCart = BrandCart(
            token = Token.generate<TokenType.BRAND_CART>().id,
            brandToken = brandToken.id,
            state = state,
            requestedShipDate = requestedShipDate?.millis,
            lastUpdatedByRetailerAt = 1700000000499L,
            lastItemAddedAt = 1700000000499L,
            eligibleForInsider = false,
            fulfilledByFaireBenefitsType = fulfilledByFaireBenefitsType,
        )

        return BrandCartWithoutItemsField(brandCart)
    }
}
